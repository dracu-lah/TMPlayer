package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.tmplayer.data.ChatBrief
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FormFactor
import com.tmplayer.data.GlobalSearch
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ResultGroup
import com.tmplayer.data.SearchFilters
import com.tmplayer.data.SearchKind
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.Tv
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The search page after the SRCH pass (2026-12-06), per form factor, into `design/search-ux/` for
 * its index.html: the best match on top, the groups with their counts, the suggestions as you type,
 * one row of filter chips with Clear filters while one is on. Each shot also checks those parts are
 * there, so it is a test and not only a picture.
 */
private object Ux {
    val chats = listOf(
        ChatSummary(1, "Harbour Lights fans", null, 0, ChatKind.Group),
        ChatSummary(2, "Weekend Club", null, 0, ChatKind.Channel),
        ChatSummary(3, "Harbour photos", null, 0, ChatKind.Channel),
    )

    fun video(id: Long, name: String, chat: Long = 1) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900_000_000, durationSec = 5_400,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = (1000 - id).toInt(), fileName = name,
    )

    val groups = listOf(
        ResultGroup("video:1", listOf(video(1, "Harbour.2020.1080p.mkv"), video(11, "Harbour.2020.720p.mkv", 3))),
        ResultGroup("video:3", listOf(video(3, "Night Harbour 2021 1080p.mkv", 2))),
        ResultGroup("video:4", listOf(video(4, "Harbour at Dawn 2019 2160p.mkv", 2))),
        ResultGroup("video:5", listOf(video(5, "Harbour Notes 2018 720p.mkv", 3))),
    )

    fun state(q: String = "harbour") = GlobalSearchState(
        query = GlobalSearch.parse(q),
        groups = groups,
        chats = chats.associate { it.id to ChatBrief.of(it) },
        endReached = true,
        suggestions = listOf("Harbour Lights", "Harbour at Dawn", "Night Harbour"),
        filters = SearchFilters(kind = SearchKind.Videos),
    )

    fun save(name: String, bitmap: Bitmap) {
        val file = File("../design/search-ux/$name").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

@OptIn(ExperimentalTestApi::class)
abstract class TouchUxShots {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        Motion.reduced = false
    }

    protected fun shot(name: String, text: String = "harbour", state: GlobalSearchState = Ux.state(text)) {
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                var field by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
                PhoneSearchScreen(
                    state = state.copy(query = GlobalSearch.parse(field.text)),
                    text = field,
                    onText = { field = it },
                    onSubmit = {},
                    onClose = {},
                    fieldModifier = Modifier,
                    chats = Ux.chats,
                    favourites = setOf(2L),
                    recentSearches = listOf("harbour lights", "night harbour"),
                    continueWatching = emptyList(),
                    continueArt = { it.toMediaItem() },
                    progress = { null },
                    onOpenChat = {},
                    onOpenGroup = {},
                    onResume = {},
                    onFilters = {},
                    onSort = {},
                    onLoadMore = {},
                    onRetry = {},
                    onRemoveRecent = {},
                    onClearRecent = { emptyList() },
                    onRestoreRecent = {},
                    onVoice = {},
                    listState = rememberLazyListState(),
                )
            }
        }
        rule.waitForIdle()
        repeat(5) { rule.mainClock.advanceTimeBy(100) }
        if (text.isNotBlank()) {
            // The group heading and the sort chip.
            rule.onAllNodesWithText("Best match").assertCountEquals(2)
            rule.onNodeWithText("Videos in your chats (3)").assertExists()
            rule.onNodeWithTag("search-clear-filters").assertExists()
            rule.onNodeWithText("Harbour Lights").assertExists()
        }
        Ux.save(name, rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap())
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-port-night-xxhdpi")
class SearchUxPhone360Shots : TouchUxShots() {
    @Test fun results() = shot("phone-360-results.png")
    @Test fun empty() = shot("phone-360-empty.png", text = "", state = GlobalSearchState())
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-port-night-xxhdpi")
class SearchUxPhone393Shots : TouchUxShots() {
    @Test fun results() = shot("phone-393-results.png")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w800dp-h1280dp-port-night-mdpi")
class SearchUxTabletPortraitShots : TouchUxShots() {
    @Test fun results() = shot("tablet-800x1280-results.png")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-mdpi")
class SearchUxTabletLandscapeShots : TouchUxShots() {
    @Test fun results() = shot("tablet-1280x800-results.png")
}

@OptIn(ExperimentalTestApi::class)
abstract class TvUxShots {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    protected fun shot(name: String) {
        FormFactor.override(true)
        Motion.reduced = true
        rule.setContent {
            TMPlayerTheme {
                var words by remember { mutableStateOf("harbour") }
                Column(Modifier.fillMaxSize().background(Tone.background).padding(top = TV_BAR_HEIGHT, end = Tv.SafeH)) {
                    TvSearchScreen(
                        state = Ux.state().copy(query = GlobalSearch.parse(words)),
                        text = words,
                        onText = { words = it },
                        onSubmit = {},
                        chats = Ux.chats,
                        favourites = setOf(2L),
                        recentSearches = emptyList(),
                        suggestions = emptyList(),
                        progress = { null },
                        onOpenChat = {},
                        onOpenGroup = {},
                        onFilters = {},
                        onSort = {},
                        onLoadMore = {},
                        onRetry = {},
                    )
                }
            }
        }
        rule.waitForIdle()
        repeat(5) { rule.mainClock.advanceTimeBy(100) }
        rule.onNodeWithTag("search-clear-filters").assertExists()
        rule.onAllNodesWithTag("search-suggestion").assertCountEquals(3)
        Ux.save(name, rule.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap())
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-tvdpi")
class SearchUxTv720Shots : TvUxShots() {
    @Test fun results() = shot("tv-720p-results.png")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class SearchUxTv1080Shots : TvUxShots() {
    @Test fun results() = shot("tv-1080p-results.png")
}
